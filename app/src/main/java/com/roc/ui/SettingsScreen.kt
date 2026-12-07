package com.roc.ui

import android.Manifest
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.roc.data.DataIO
import com.roc.data.LocationDb
import com.roc.data.Place
import com.roc.data.Prefs
import com.roc.data.TrackingState
import com.roc.service.TrackingService
import com.roc.service.SummaryNotifier
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val db = remember { LocationDb.get(ctx) }
    val scope = rememberCoroutineScope()
    val running by TrackingState.running.collectAsState()
    val startTracking = rememberStartTracking()

    var smart by remember { mutableStateOf(Prefs.smart(ctx)) }
    var movingSec by remember { mutableIntStateOf(Prefs.movingSec(ctx)) }
    var stillMin by remember { mutableIntStateOf(Prefs.stillMin(ctx)) }
    var bgGranted by remember { mutableStateOf(TrackingService.hasBackgroundPermission(ctx)) }
    var batteryOk by remember { mutableStateOf(isIgnoringBattery(ctx)) }
    var count by remember { mutableLongStateOf(0L) }
    var since by remember { mutableStateOf<Long?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        bgGranted = TrackingService.hasBackgroundPermission(ctx)
        batteryOk = isIgnoringBattery(ctx)
    }
    LaunchedEffect(reload) {
        val (c, f) = withContext(Dispatchers.IO) { db.count() to db.firstTime() }
        count = c; since = f
    }
    var places by remember { mutableStateOf<List<Place>>(emptyList()) }
    var openPlace by remember { mutableStateOf<Place?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(reload) { places = withContext(Dispatchers.IO) { db.places() } }

    var backupPassword by remember { mutableStateOf<String?>(null) }
    var askBackup by remember { mutableStateOf(false) }
    var plainWarn by remember { mutableStateOf(false) }
    var importUri by remember { mutableStateOf<android.net.Uri?>(null) }

    fun runImport(uri: android.net.Uri, password: String?) {
        scope.launch {
            busy = "İçe aktarılıyor… (büyük dosyalarda birkaç dakika sürebilir)"
            val res = withContext(Dispatchers.IO) {
                try { DataIO.import(ctx, uri, db, password) }
                catch (_: DataIO.WrongPassword) { DataIO.Result(-1, 0) }
                catch (_: Exception) { null }
            }
            busy = null
            reload++
            Toast.makeText(
                ctx,
                when {
                    res == null -> "Dosya okunamadı"
                    res.read == -1 -> "Parola yanlış"
                    res.read == 0 -> "Dosyada konum kaydı bulunamadı"
                    else -> String.format(TR, "%,d kayıt okundu, %,d yeni kayıt eklendi", res.read, res.added)
                },
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val pw = backupPassword
        backupPassword = null
        if (uri != null) scope.launch {
            busy = "Yedekleniyor…"
            val ok = withContext(Dispatchers.IO) {
                try { DataIO.writeBackup(ctx, uri, db, pw); true } catch (_: Exception) { false }
            }
            busy = null
            Toast.makeText(ctx, if (ok) "Yedek kaydedildi" else "Yedek kaydedilemedi", Toast.LENGTH_LONG).show()
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val encrypted = withContext(Dispatchers.IO) { DataIO.isEncrypted(ctx, uri) }
            if (encrypted) importUri = uri else runImport(uri, null)
        }
    }
    val bgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        bgGranted = TrackingService.hasBackgroundPermission(ctx)
    }

    fun reconfigure() { if (running) TrackingService.start(ctx, reconfigure = true) }

    var showIntervals by remember { mutableStateOf(false) }
    var exportPick by remember { mutableStateOf(false) }
    var notifOk by remember { mutableStateOf(notificationsAllowed(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { notifOk = notificationsAllowed(ctx) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text("Ayarlar", Modifier.padding(start = 20.dp, top = 20.dp, bottom = 12.dp), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)

        // ---------- Durum kartı ----------
        androidx.compose.material3.Card(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = if (running) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
            )
        ) {
            Column(Modifier.padding(vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Konum kaydı", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (running) "Açık · bildirimden de durdurabilirsin" else "Kapalı",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Switch(checked = running, onCheckedChange = { if (it) startTracking() else TrackingService.stop(ctx) })
                }
                val problems = buildList {
                    if (!bgGranted && Build.VERSION.SDK_INT >= 29) add(Triple("Arka planda konum izni yok", "İzin ver") {
                        if (!TrackingService.hasLocationPermission(ctx)) {
                            Toast.makeText(ctx, "Önce kaydı başlatıp konum izni ver", Toast.LENGTH_SHORT).show()
                        } else bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    })
                    if (!batteryOk) add(Triple("Pil optimizasyonu kaydı durdurabilir", "Kapat") { requestIgnoreBattery(ctx) })
                    if (!notifOk) add(Triple("Bildirimler kapalı", "Aç") { openNotificationSettings(ctx) })
                }
                androidx.compose.material3.HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                if (problems.isEmpty()) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Icon(Icons.Outlined.CheckCircle, null, tint = androidx.compose.ui.graphics.Color(0xFF22C55E))
                        Spacer(Modifier.width(10.dp))
                        Text("Arka planda kesintisiz çalışmaya hazır", style = MaterialTheme.typography.bodyMedium)
                    }
                } else problems.forEach { (text, action, fix) ->
                    Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Icon(Icons.Outlined.WarningAmber, null, tint = androidx.compose.ui.graphics.Color(0xFFF59E0B))
                        Spacer(Modifier.width(10.dp))
                        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = fix) { Text(action) }
                    }
                }
            }
        }

        // ---------- Kayıt ----------
        Section("Kayıt")
        ListItem(
            headlineContent = { Text("Akıllı pil modu") },
            supportingContent = { Text("Dururken seyrek, hareket ederken sık kayıt") },
            trailingContent = { Switch(checked = smart, onCheckedChange = { smart = it; Prefs.setSmart(ctx, it); reconfigure() }) }
        )
        ListItem(
            headlineContent = { Text("Kayıt sıklığı") },
            supportingContent = { Text("Hareket halinde $movingSec sn" + if (smart) " · sabitken $stillMin dk" else "") },
            trailingContent = { Icon(if (showIntervals) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null) },
            modifier = Modifier.clickableItem { showIntervals = !showIntervals }
        )
        androidx.compose.animation.AnimatedVisibility(showIntervals) {
            Column {
                Label("Hareket halindeyken")
                Segments(listOf(10, 15, 30, 60), movingSec, { "$it sn" }) {
                    movingSec = it; Prefs.setMovingSec(ctx, it); reconfigure()
                }
                if (smart) {
                    Label("Sabitken")
                    Segments(listOf(2, 5, 10, 15), stillMin, { "$it dk" }) {
                        stillMin = it; Prefs.setStillMin(ctx, it); reconfigure()
                    }
                }
                Text(
                    "Sık kayıt daha düzgün rota, seyrek kayıt daha az pil demek.",
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Section("Akıllı özellikler")
        SmartSettings(onChanged = { reconfigure() })

        Section("Gizlilik")
        PrivacySettings()

        Section("Bildirimler")
        NotificationSettings(onChanged = { reconfigure() })

        if (places.isNotEmpty()) {
            Section("Yerlerim")
            places.forEach { pl ->
                ListItem(
                    leadingContent = { Icon(Icons.Outlined.Place, null) },
                    headlineContent = { Text(pl.name) },
                    supportingContent = { Text("Geliş-çıkış geçmişi") },
                    modifier = Modifier.clickableItem { openPlace = pl }
                )
            }
        }

        Section("Veriler")
        Text(
            (if (count == 0L) "Henüz kayıt yok" else String.format(TR, "%,d kayıt", count)) +
                (since?.let { " · " + DateTimeFormatter.ofPattern("d MMMM yyyy", TR).format(Instant.ofEpochMilli(it).atZone(zone)) + " tarihinden beri" } ?: "") +
                " · yalnızca bu telefonda, şifreli",
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        ListItem(
            leadingContent = { Icon(Icons.Outlined.Backup, null) },
            headlineContent = { Text("Yedek al") },
            supportingContent = { Text("İstersen parolayla şifrelenir") },
            modifier = Modifier.clickableItem { askBackup = true }
        )
        ListItem(
            leadingContent = { Icon(Icons.Outlined.Restore, null) },
            headlineContent = { Text("Geri yükle / içe aktar") },
            supportingContent = { Text("Yedek, GPX ya da Google Zaman Çizelgesi dosyası") },
            modifier = Modifier.clickableItem { importLauncher.launch(arrayOf("*/*")) }
        )
        ListItem(
            leadingContent = { Icon(Icons.Outlined.FileDownload, null) },
            headlineContent = { Text("Dışa aktar") },
            supportingContent = { Text("GPX (harita uygulamaları) ya da CSV (Excel)") },
            modifier = Modifier.clickableItem { exportPick = true }
        )
        ListItem(
            leadingContent = { Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
            headlineContent = { Text("Tüm verileri sil", color = MaterialTheme.colorScheme.error) },
            modifier = Modifier.clickableItem { confirmDelete = true }
        )
        Spacer(Modifier.height(24.dp))
    }

    if (exportPick) {
        AlertDialog(
            onDismissRequest = { exportPick = false },
            title = { Text("Dışa aktar") },
            text = { Text("GPX: Google Earth, OsmAnd, Strava gibi harita uygulamaları için.\nCSV: Excel ya da Google E-Tablolar için.") },
            confirmButton = {
                Row {
                    TextButton(onClick = { exportPick = false; scope.launch { export(ctx, db, gpx = true) } }) { Text("GPX") }
                    TextButton(onClick = { exportPick = false; scope.launch { export(ctx, db, gpx = false) } }) { Text("CSV") }
                }
            },
            dismissButton = { TextButton(onClick = { exportPick = false }) { Text("Vazgeç") } }
        )
    }

    openPlace?.let { pl ->
        VisitsSheet(
            pl.lat, pl.lon, pl,
            onOpenDay = { day -> openPlace = null; com.roc.data.NavBus.openDay.value = day },
            onName = {},
            onDeletePlace = { p ->
                openPlace = null
                scope.launch { withContext(Dispatchers.IO) { db.deletePlace(p.id) }; reload++ }
            },
            onDismiss = { openPlace = null }
        )
    }
    if (askBackup) {

        PasswordDialog(
            title = "Yedeği şifrele",
            message = "Parola koyarsan yedek AES-256 ile şifrelenir ve yalnızca bu parolayla geri yüklenebilir. Parolayı unutursan yedek açılamaz. Boş bırakırsan düz CSV olarak kaydedilir.",
            confirm = "Devam",
            allowEmpty = true,
            confirmTwice = true,
            onConfirm = { pw ->
                askBackup = false
                if (pw.isEmpty()) { plainWarn = true; return@PasswordDialog }
                backupPassword = pw.ifEmpty { null }
                backupLauncher.launch("roc-yedek-${LocalDate.now()}" + if (pw.isEmpty()) ".csv" else ".roc")
            },
            onDismiss = { askBackup = false }
        )
    }
    if (plainWarn) AlertDialog(
        onDismissRequest = { plainWarn = false },
        icon = { Icon(Icons.Outlined.Lock, null) },
        title = { Text("Şifresiz yedek") },
        text = { Text("Parolasız yedek düz metindir: dosyayı bulan herkes nerede, ne zaman bulunduğunu görebilir. Buluta ya da mesajla göndereceksen parola koy.") },
        confirmButton = { TextButton(onClick = {
            plainWarn = false; backupPassword = null
            backupLauncher.launch("roc-yedek-${LocalDate.now()}.csv")
        }) { Text("Yine de şifresiz") } },
        dismissButton = { TextButton(onClick = { plainWarn = false; askBackup = true }) { Text("Parola koy") } }
    )
    importUri?.let { uri ->
        PasswordDialog(
            title = "Şifreli yedek",
            message = "Bu yedek parolayla şifrelenmiş. Parolayı gir.",
            confirm = "Geri yükle",
            onConfirm = { pw -> importUri = null; runImport(uri, pw) },
            onDismiss = { importUri = null }
        )
    }
    busy?.let { msg ->
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            text = {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.padding(end = 16.dp))
                    Text(msg)
                }
            }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Tüm veriler silinsin mi?") },
            text = { Text("$count konum kaydı kalıcı olarak silinecek. Bu işlem geri alınamaz.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { withContext(Dispatchers.IO) { db.deleteAll() }; reload++ }
                }) { Text("Sil", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Vazgeç") } }
        )
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title, Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
private fun Label(text: String) = Text(
    text, Modifier.padding(start = 16.dp, top = 8.dp, bottom = 6.dp),
    style = MaterialTheme.typography.bodyMedium
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Segments(options: List<Int>, selected: Int, label: (Int) -> String, onSelect: (Int) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        options.forEachIndexed { i, v ->
            SegmentedButton(
                selected = v == selected,
                onClick = { onSelect(v) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size)
            ) { Text(label(v)) }
        }
    }
}

private fun Modifier.clickableItem(onClick: () -> Unit) = clickable(onClick = onClick)

private fun isIgnoringBattery(ctx: Context) =
    ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

@SuppressLint("BatteryLife")
private fun requestIgnoreBattery(ctx: Context) {
    try {
        ctx.startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
        )
    } catch (_: Exception) {
        ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }
}

private suspend fun export(ctx: Context, db: LocationDb, gpx: Boolean) {
    val file = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "exports").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val f = File(dir, "roc-" + LocalDate.now() + if (gpx) ".gpx" else ".csv")
        f.bufferedWriter().use { w -> if (gpx) DataIO.writeGpx(db, w) else DataIO.writeCsv(db, w) }
        f
    }
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = if (gpx) "application/gpx+xml" else "text/csv"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    ctx.startActivity(Intent.createChooser(send, "Dışa aktar").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotificationSettings(onChanged: () -> Unit) {
    val ctx = LocalContext.current
    var detail by remember { mutableStateOf(Prefs.notifDetail(ctx)) }
    var daily by remember { mutableStateOf(Prefs.dailySummary(ctx)) }
    var weekly by remember { mutableStateOf(Prefs.weeklySummary(ctx)) }
    var minute by remember { mutableIntStateOf(Prefs.summaryMinute(ctx)) }
    var warn by remember { mutableStateOf(Prefs.warnNoFix(ctx)) }
    var pickTime by remember { mutableStateOf(false) }
    var granted by remember { mutableStateOf(notificationsAllowed(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = notificationsAllowed(ctx) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = notificationsAllowed(ctx) }
    fun ensurePermission() {
        if (!granted && Build.VERSION.SDK_INT >= 33) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    if (false) {
        ListItem(
            headlineContent = { Text("Bildirimler kapalı", color = MaterialTheme.colorScheme.error) },
            supportingContent = { Text("Özetleri ve uyarıları görebilmek için bildirim izni gerekli") },
            trailingContent = {
                TextButton(onClick = {
                    if (Build.VERSION.SDK_INT >= 33) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else openNotificationSettings(ctx)
                }) { Text("Aç") }
            }
        )
    }
    ListItem(
        headlineContent = { Text("Kayıt bildiriminde günün özeti") },
        supportingContent = { Text("\"Bugün 12,4 km · Hareket halinde\" gibi") },
        trailingContent = { Switch(detail, { detail = it; Prefs.setNotifDetail(ctx, it); onChanged() }) }
    )
    ListItem(
        headlineContent = { Text("Günlük özet") },
        supportingContent = { Text("Her akşam: toplam yol, durak sayısı, en uzun durak") },
        trailingContent = {
            Switch(daily, {
                daily = it; Prefs.setDailySummary(ctx, it); SummaryNotifier.schedule(ctx)
                if (it) ensurePermission()
            })
        }
    )
    ListItem(
        headlineContent = { Text("Haftalık özet") },
        supportingContent = { Text("Pazar akşamı: haftanın km'si ve yeni yerler") },
        trailingContent = {
            Switch(weekly, {
                weekly = it; Prefs.setWeeklySummary(ctx, it); SummaryNotifier.schedule(ctx)
                if (it) ensurePermission()
            })
        }
    )
    if (daily || weekly) {
        ListItem(
            headlineContent = { Text("Özet saati") },
            trailingContent = { TextButton(onClick = { pickTime = true }) { Text(fmtMinute(minute)) } },
            modifier = Modifier.clickableItem { pickTime = true }
        )
        ListItem(
            headlineContent = { Text("Örnek gönder") },
            supportingContent = { Text("Bugünün özetini şimdi bildirim olarak göster") },
            modifier = Modifier.clickableItem {
                ensurePermission()
                Thread { SummaryNotifier.postDaily(ctx) }.start()
            }
        )
    }
    var more by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(if (more) "Daha az" else "Diğer bildirim ayarları") },
        trailingContent = { Icon(if (more) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null) },
        modifier = Modifier.clickableItem { more = !more }
    )
    if (more) ListItem(
        headlineContent = { Text("Konum alınamazsa uyar") },
        supportingContent = { Text("15 dk boyunca konum gelmezse (konum kapalı, GPS yok)") },
        trailingContent = { Switch(warn, { warn = it; Prefs.setWarnNoFix(ctx, it) }) }
    )
    if (more) ListItem(
        headlineContent = { Text("Sistem bildirim ayarları") },
        supportingContent = { Text("Ses, titreşim ve kanal ayarları") },
        modifier = Modifier.clickableItem { openNotificationSettings(ctx) }
    )

    if (pickTime) {
        val st = rememberTimePickerState(minute / 60, minute % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            text = { TimePicker(st) },
            confirmButton = {
                TextButton(onClick = {
                    minute = st.hour * 60 + st.minute
                    Prefs.setSummaryMinute(ctx, minute); SummaryNotifier.schedule(ctx); pickTime = false
                }) { Text("Tamam") }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Vazgeç") } }
        )
    }
}

private fun notificationsAllowed(ctx: Context) =
    androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled()

private fun openNotificationSettings(ctx: Context) {
    try {
        ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
    } catch (_: Exception) {}
}

@Composable
fun PasswordDialog(
    title: String, message: String, confirm: String,
    allowEmpty: Boolean = false, confirmTwice: Boolean = false,
    onConfirm: (String) -> Unit, onDismiss: () -> Unit,
) {
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    val mismatch = confirmTwice && pw.isNotEmpty() && pw != pw2
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(message, style = MaterialTheme.typography.bodyMedium)
                androidx.compose.material3.OutlinedTextField(
                    pw, { pw = it }, label = { Text("Parola") }, singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password)
                )
                if (confirmTwice && pw.isNotEmpty()) androidx.compose.material3.OutlinedTextField(
                    pw2, { pw2 = it }, label = { Text("Parola (tekrar)") }, singleLine = true, isError = mismatch,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password)
                )
                if (mismatch) Text("Parolalar aynı değil", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(pw) }, enabled = (allowEmpty || pw.isNotEmpty()) && !mismatch) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrivacySettings() {
    val ctx = LocalContext.current
    val act = ctx as androidx.fragment.app.FragmentActivity
    var lock by remember { mutableStateOf(Prefs.lockEnabled(ctx) && AppLock.available(act)) }
    var geo by remember { mutableStateOf(Prefs.geocode(ctx)) }
    ListItem(
        leadingContent = { Icon(Icons.Outlined.Place, null) },
        headlineContent = { Text("Adresleri göster") },
        supportingContent = { Text("Durakların sokak/mahalle adı için koordinatlar Google'ın adres servisine gider. Kapalıyken sadece verdiğin isimler ve koordinat görünür.") },
        trailingContent = { Switch(geo, { geo = it; Prefs.setGeocode(ctx, it) }) }
    )
    var after by remember { mutableIntStateOf(Prefs.lockAfterSec(ctx)) }
    ListItem(
        leadingContent = { Icon(Icons.Outlined.Lock, null) },
        headlineContent = { Text("Uygulama kilidi") },
        supportingContent = { Text("Açılışta parmak izi, yüz ya da ekran kilidi (PIN/desen) ister") },
        trailingContent = {
            Switch(lock, { want ->
                if (!AppLock.available(act)) {
                    Toast.makeText(ctx, "Önce telefonda bir ekran kilidi ya da parmak izi ayarla", Toast.LENGTH_LONG).show()
                    return@Switch
                }
                // Açarken de kapatırken de kimlik doğrula
                AppLock.authenticate(act, if (want) "Kilidi aç" else "Kilidi kapat") {
                    lock = want; Prefs.setLockEnabled(ctx, want)
                    (act as? MainActivity)?.applyRecentsPrivacy()
                }
            })
        }
    )
    if (lock) {
        Label("Arka plandan dönünce kilitle")
        Segments(listOf(0, 60, 300, 900), after, { if (it == 0) "Hemen" else "${it / 60} dk" }) {
            after = it; Prefs.setLockAfterSec(ctx, it)
        }
    }
    ListItem(
        leadingContent = { Icon(Icons.Outlined.Shield, null) },
        headlineContent = { Text("Veriler şifreli") },
        supportingContent = {
            Text("AES-256 · anahtar telefonun güvenli donanımında")
        }
    )
}


@Composable
private fun SmartSettings(onChanged: () -> Unit) {
    val ctx = LocalContext.current
    var memory by remember { mutableStateOf(Prefs.placeMemory(ctx)) }
    var steps by remember { mutableStateOf(Prefs.steps(ctx)) }
    var phone by remember { mutableStateOf(Prefs.safePhone(ctx)) }
    var fromH by remember { mutableIntStateOf(Prefs.safeFromHour(ctx)) }
    var health by remember { mutableStateOf(false) }
    val stepPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        steps = ok; Prefs.setSteps(ctx, ok); onChanged()
    }
    val smsPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    ListItem(
        headlineContent = { Text("Yer hatırlatıcısı") },
        supportingContent = { Text("Bir yere uzun aradan sonra gelince son ziyaretini ve notunu hatırlatır") },
        trailingContent = { Switch(memory, { memory = it; Prefs.setPlaceMemory(ctx, it) }) }
    )
    ListItem(
        headlineContent = { Text("Adım sayacı") },
        supportingContent = { Text("Telefonun sensöründen günlük adımları kaydeder") },
        trailingContent = { Switch(steps, { want ->
            if (want && android.os.Build.VERSION.SDK_INT >= 29 &&
                androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.ACTIVITY_RECOGNITION) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) stepPerm.launch(android.Manifest.permission.ACTIVITY_RECOGNITION)
            else { steps = want; Prefs.setSteps(ctx, want); onChanged() }
        }) }
    )
    ListItem(
        headlineContent = { Text("Eve güvenli varış SMS'i") },
        supportingContent = {
            Column {
                Text("Saat $fromH:00'dan sonra eve varınca bu numaraya bir kez \"Eve vardım\" mesajı gider. Boş bırakırsan kapalı.")
                OutlinedTextField(phone, { v ->
                    phone = v.filter { it.isDigit() || it == '+' || it == ' ' }; Prefs.setSafePhone(ctx, phone.trim())
                }, Modifier.fillMaxWidth().padding(top = 6.dp), singleLine = true, label = { Text("Telefon") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone),
                    trailingIcon = {
                        if (phone.isNotBlank() && androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.SEND_SMS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                            TextButton(onClick = { smsPerm.launch(android.Manifest.permission.SEND_SMS) }) { Text("İzin ver") }
                    })
                Segments(listOf(20, 21, 22, 23), fromH, { "$it:00" }) { fromH = it; Prefs.setSafeFromHour(ctx, it) }
            }
        }
    )
    ListItem(
        headlineContent = { Text("Kayıt sağlığı") },
        supportingContent = { Text("Son 14 günde ne kadar kayıt alındı, boşluklar neden oldu") },
        modifier = Modifier.clickable { health = true }
    )
    if (health) RecordHealthSheet { health = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecordHealthSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val db = remember { LocationDb.get(ctx) }
    class Day(val date: java.time.LocalDate, val cover: Float, val gaps: List<Triple<Long, Long, String>>)
    var days by remember { mutableStateOf<List<Day>?>(null) }
    LaunchedEffect(Unit) {
        days = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val zone = java.time.ZoneId.systemDefault()
            val now = System.currentTimeMillis()
            (0L until 14L).map { i ->
                val d = java.time.LocalDate.now().minusDays(i)
                val from = d.atStartOfDay(zone).toInstant().toEpochMilli()
                val to = minOf(d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), now)
                val ts = db.between(from, to).map { it.t }
                val ev = db.events(from - 6 * 3_600_000L, to)
                val gapMs = 45 * 60_000L
                val edges = listOf(from) + ts + listOf(to)
                var missing = 0L
                val gaps = ArrayList<Triple<Long, Long, String>>()
                for (k in 1 until edges.size) {
                    val a = edges[k - 1]; val b = edges[k]
                    if (b - a > gapMs) {
                        missing += b - a
                        // Durağanken seyrek kayıt normal; sadece başında/sonunda veri olmayan uzun boşlukları raporla
                        val inside = ev.filter { it.first in (a - 60_000)..b }.map { it.second }
                        val reason = when {
                            "boot" in inside -> "Telefon yeniden başlatıldı"
                            "stop" in inside -> "Kaydı durdurdun"
                            "no_fix" in inside -> "Konum alınamadı"
                            "killed" in inside -> "Sistem uygulamayı durdurdu"
                            ts.isEmpty() || k == 1 || k == edges.size - 1 -> "Kayıt yok · sistem uygulamayı durdurmuş olabilir"
                            else -> "Sabit kalındı ya da kayıt seyrekleşti"
                        }
                        if (b - a > 2 * 3_600_000L || !reason.startsWith("Sabit")) gaps += Triple(a, b, reason)
                    }
                }
                val span = (to - from).coerceAtLeast(1)
                Day(d, (1f - missing.toFloat() / span).coerceIn(0f, 1f), gaps)
            }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text("Kayıt sağlığı", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("Sabit dururken seyrek kayıt normaldir; uzun boşluklar listelenir.", Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val l = days
        if (l == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp))
        else androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().heightIn(max = 560.dp).padding(horizontal = 20.dp)) {
            items(l.size) { i ->
                val d = l[i]
                val tf = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
                val z = java.time.ZoneId.systemDefault()
                Column(Modifier.padding(vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(java.time.format.DateTimeFormatter.ofPattern("d MMM EEE", java.util.Locale.forLanguageTag("tr")).format(d.date), Modifier.width(96.dp),
                            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        LinearProgressIndicator(progress = { d.cover }, Modifier.weight(1f).height(8.dp),
                            color = if (d.cover > 0.8f) Color(0xFF34D399) else if (d.cover > 0.5f) Color(0xFFFBBF24) else Color(0xFFF87171))
                        Text(" %${(d.cover * 100).toInt()}", style = MaterialTheme.typography.labelMedium)
                    }
                    for ((a, b, r) in d.gaps) Text(
                        tf.format(java.time.Instant.ofEpochMilli(a).atZone(z)) + "–" + tf.format(java.time.Instant.ofEpochMilli(b).atZone(z)) + " · " + r,
                        Modifier.padding(start = 96.dp, top = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
