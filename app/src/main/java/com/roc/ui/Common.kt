package com.roc.ui

import android.Manifest
import android.content.Context
import android.location.Geocoder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.roc.service.TrackingService
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Biçimlendirme dili: cihaz dili (tarih, ay adları, sayılar). */
val TR: Locale get() = Locale.getDefault()

fun weekdayShort(): List<String> = java.time.DayOfWeek.entries.map { it.getDisplayName(java.time.format.TextStyle.SHORT, TR).trimEnd('.') }
fun monthInitials(): List<String> = java.time.Month.entries.map { it.getDisplayName(java.time.format.TextStyle.NARROW, TR) }
val zone: ZoneId get() = ZoneId.systemDefault()

fun LocalDate.startMs() = atStartOfDay(zone).toInstant().toEpochMilli()
fun Long.toLocalTime() = Instant.ofEpochMilli(this).atZone(zone).toLocalTime()

private val hm = DateTimeFormatter.ofPattern("HH:mm", TR)
fun fmtTime(ms: Long): String = hm.format(ms.toLocalTime())

/** Tam sayı: "92 km" / "57 mi". */
fun fmtDistanceShort(m: Double): String = if (Units.miles) "${(m / 1609.34).toInt()} mi" else "${(m / 1000).toInt()} km"

object Units { @Volatile var miles = false }

fun fmtDistance(m: Double): String = if (Units.miles) when {
    m < 160.9 -> "${(m * 3.28084).toInt()} ft"
    m < 160_934 -> String.format(TR, "%.1f mi", m / 1609.34)
    else -> String.format(TR, "%,d mi", (m / 1609.34).toInt())
} else when {
    m < 1000 -> "${m.toInt()} m"
    m < 100_000 -> String.format(TR, "%.1f km", m / 1000)
    else -> String.format(TR, "%,d km", (m / 1000).toInt())
}

fun fmtDuration(ms: Long): String {
    val min = ms / 60_000
    val h = min / 60
    return when {
        h >= 1 && min % 60 > 0 -> "$h sa ${min % 60} dk"
        h >= 1 -> "$h sa"
        else -> "$min dk"
    }
}

fun fmtHours(minutes: Float): String =
    if (minutes < 90) "${minutes.toInt()} dk" else String.format(TR, L("%.0f saat"), minutes / 60)

/** İzinleri isteyip servisi başlatan fonksiyon döndürür. */
@Composable
fun rememberStartTracking(): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (TrackingService.hasLocationPermission(ctx)) TrackingService.start(ctx)
    }
    return {
        val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
        launcher.launch(perms.toTypedArray())
    }
}

/** Koordinattan kısa adres (ağ gerekir, olmazsa null). IO iş parçacığında çağırın. */
@Suppress("DEPRECATION")
fun shortAddress(ctx: Context, lat: Double, lon: Double): String? = try {
    if (!Geocoder.isPresent() || !com.roc.data.Prefs.geocode(ctx)) null
    else Geocoder(ctx, TR).getFromLocation(lat, lon, 1)?.firstOrNull()?.let { a ->
        // "İsimsiz Yol" / "Unnamed Road" yerine mahalle ve ilçe
        val street = a.thoroughfare?.takeUnless { it.contains(L("İsimsiz"), true) || it.contains("Unnamed", true) }
        val area = a.subLocality ?: a.locality ?: a.subAdminArea
        val town = a.subAdminArea ?: a.locality
        val parts = if (street != null) listOfNotNull(street, area) else listOfNotNull(area, town)
        parts.distinct().joinToString(", ").ifBlank { null }
    }
} catch (_: Exception) { null }

@Composable
fun StatCard(label: String, value: String, modifier: Modifier = Modifier, sub: String? = null) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            val big = value.length <= 7
            Text(value, style = if (big) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
                overflow = androidx.compose.ui.text.style.TextOverflow.Clip)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}


/** Tema seçimi (Ayarlar'dan değişince hemen uygulanır). */
object ThemeMode { val mode = androidx.compose.runtime.mutableStateOf("system") }

@androidx.compose.runtime.Composable
fun rocDark(): Boolean = when (ThemeMode.mode.value) {
    "dark" -> true
    "light" -> false
    else -> androidx.compose.foundation.isSystemInDarkTheme()
}
