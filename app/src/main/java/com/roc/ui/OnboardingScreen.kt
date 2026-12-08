package com.roc.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.roc.R
import com.roc.data.DataIO
import com.roc.data.LocationDb
import com.roc.data.Prefs
import com.roc.service.TrackingService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** İlk açılış: karşılama → konum ve pil → geçmişi getir. */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp)) {
            // İlerleme
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(3) { i ->
                    Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp))
                        .then(Modifier.padding(0.dp))) {
                        LinearProgressIndicator(progress = { if (i <= step) 1f else 0f }, Modifier.fillMaxSize(), drawStopIndicator = {})
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                when (step) {
                    0 -> Welcome { step = 1 }
                    1 -> LocationBattery(onNext = { step = 2 })
                    else -> ImportHistory(onDone)
                }
            }
        }
    }
}

@Composable
private fun Welcome(onNext: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
        Image(painterResource(R.drawable.ic_launcher_fg), null, Modifier.size(140.dp).clip(RoundedCornerShape(40.dp)).align(Alignment.CenterHorizontally))
        Text(L("Nerede olduğunu hatırla.\nKimseyle paylaşmadan."), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(24.dp))
        Bullet(Icons.Outlined.CloudOff, L("Sunucu yok, hesap yok, reklam yok. Konum geçmişin sadece bu telefonda, şifreli durur."))
        Bullet(Icons.Outlined.VolunteerActivism, L("Tamamen ücretsiz. Hiçbir özellik kilitli değil."))
        Bullet(Icons.Outlined.IosShare, L("İstediğin an dışa aktar ya da tamamen sil."))
        Spacer(Modifier.height(32.dp))
        Button(onNext, Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp)) { Text(L("Başla")) }
    }
}

@Composable
private fun LocationBattery(onNext: () -> Unit) {
    val ctx = LocalContext.current
    var fine by remember { mutableStateOf(TrackingService.hasLocationPermission(ctx)) }
    var bg by remember { mutableStateOf(TrackingService.hasBackgroundPermission(ctx)) }
    val bgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { bg = TrackingService.hasBackgroundPermission(ctx) }
    val fineLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        fine = TrackingService.hasLocationPermission(ctx)
        if (fine) {
            if (Build.VERSION.SDK_INT >= 33) notifLauncherHolder?.invoke()
            if (Build.VERSION.SDK_INT >= 29 && !bg) bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    notifLauncherHolder = { if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 32.dp)) {
        Text(L("Konum ve pil"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        StepCard(Icons.Outlined.MyLocation, L("Konum izni: \"Her zaman\""),
            L("Roc, uygulama kapalıyken de gün boyu nerede olduğunu kaydedebilmek için arka planda konuma ihtiyaç duyar. Konumun telefondan hiçbir yere gönderilmez."),
            done = fine && bg, action = if (!fine) L("İzin ver") else if (!bg) L("\"Her zaman\" seç") else null) {
            if (!fine) fineLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            else if (Build.VERSION.SDK_INT >= 29) bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
        Spacer(Modifier.height(12.dp))
        val guide = batteryGuide()
        StepCard(Icons.Outlined.BatteryChargingFull, L("Pil ayarları · %1\$s", guide.first), guide.second, done = false, action = L("Pil ayarlarını aç")) {
            openBatterySettings(ctx)
        }
        Spacer(Modifier.height(28.dp))
        Button({ if (fine) TrackingService.start(ctx); onNext() }, Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp)) { Text(L("Devam")) }
        TextButton(onNext, Modifier.fillMaxWidth()) { Text(L("Sonra yaparım")) }
    }
}

private var notifLauncherHolder: (() -> Unit)? = null

@Composable
private fun ImportHistory(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            val msg = withContext(Dispatchers.IO) {
                try {
                    if (DataIO.isEncrypted(ctx, uri)) L("Şifreli yedeği Ayarlar → Yedek ve veriler'den geri yükleyebilirsin.")
                    else { val r = DataIO.import(ctx, uri, LocationDb.get(ctx)); String.format(TR, L("%,d konum eklendi"), r.added) }
                } catch (e: Exception) { e.message ?: L("Dosya okunamadı") }
            }
            busy = false
            Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
            if (msg.contains("eklendi")) finish(ctx, onDone)
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 32.dp)) {
        Text(L("Geçmişini getir"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(L("Google Haritalar Zaman Çizelgesi'ndeki geçmişini Roc'a taşıyabilirsin:"), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(12.dp))
        for ((i, t) in listOf(
            L("Telefonda Ayarlar → Konum → Konum hizmetleri → Zaman Çizelgesi'ni aç."),
            L("\"Zaman Çizelgesi verilerini dışa aktar\"a dokun ve dosyayı kaydet."),
            L("Aşağıdaki \"Dosyayı seç\" ile o dosyayı seç."),
        ).withIndex()) Row(Modifier.padding(vertical = 4.dp)) {
            Text("${i + 1}.", Modifier.width(24.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text(t, style = MaterialTheme.typography.bodyMedium)
        }
        Text(L("GPX dosyası ve Roc yedeği de olur."), Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(28.dp))
        Button({ pick.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth().height(52.dp), enabled = !busy, shape = RoundedCornerShape(16.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(L("Dosyayı seç"))
        }
        TextButton({ finish(ctx, onDone) }, Modifier.fillMaxWidth()) { Text(L("Şimdilik geç, bugünden başla")) }
    }
}

private fun finish(ctx: Context, onDone: () -> Unit) {
    Prefs.setOnboarded(ctx, true)
    if (TrackingService.hasLocationPermission(ctx)) TrackingService.start(ctx)
    onDone()
}

@Composable
private fun Bullet(icon: ImageVector, text: String) {
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun StepCard(icon: ImageVector, title: String, text: String, done: Boolean, action: String?, onAction: () -> Unit) {
    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (done) Icons.Outlined.CheckCircle else icon, null,
                    tint = if (done) androidx.compose.ui.graphics.Color(0xFF6EE7B7) else MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(8.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (action != null && !done) FilledTonalButton(onAction, Modifier.padding(top = 12.dp).heightIn(min = 44.dp)) { Text(action) }
        }
    }
}

/** Telefon markasına göre kısa pil rehberi. */
fun batteryGuide(): Pair<String, String> {
    val m = Build.MANUFACTURER.lowercase()
    return when {
        m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") -> "Xiaomi / HyperOS" to
            L("1) Otomatik başlatma: Roc'u aç.\n2) Pil tasarrufu: \"Kısıtlama yok\" seç.\n3) Son uygulamalarda Roc'u aşağı çekip kilitle.")
        m.contains("samsung") -> "Samsung" to
            L("Ayarlar → Pil → Arka plan kullanım sınırları: Roc'u \"Hiç uyutulmayan uygulamalar\"a ekle. Uygulama pil kullanımı: \"Kısıtlanmamış\".")
        m.contains("huawei") || m.contains("honor") -> "Huawei / Honor" to
            L("Pil → Uygulama başlatma: Roc için otomatik yönetimi kapat, üç seçeneği de aç.")
        m.contains("oppo") || m.contains("realme") || m.contains("oneplus") -> "OPPO / realme / OnePlus" to
            L("Uygulama bilgisi → Pil kullanımı: \"Arka planda etkinliğe izin ver\" ve \"Otomatik başlatma\"yı aç.")
        m.contains("vivo") -> "vivo" to L("Pil → Arka planda yüksek güç tüketimi: Roc'a izin ver. Otomatik başlatmayı aç.")
        else -> "Android" to L("Pil optimizasyonu listesinde Roc'u \"Optimize etme\" olarak işaretle; böylece kayıt kesilmez.")
    }
}

fun openBatterySettings(ctx: Context) {
    val m = Build.MANUFACTURER.lowercase()
    val vendor = when {
        m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") ->
            Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))
        else -> null
    }
    try { if (vendor != null) { ctx.startActivity(vendor); return } } catch (_: Exception) {}
    requestIgnoreBattery(ctx)
}
