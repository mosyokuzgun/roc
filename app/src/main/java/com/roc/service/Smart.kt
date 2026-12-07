package com.roc.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.roc.R
import com.roc.data.Home
import com.roc.data.LocationDb
import com.roc.data.Prefs
import com.roc.data.Timeline
import com.roc.ui.MainActivity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Bir yere varıldığında (servis "sabit" moda geçince) çalışır:
 *  - Zaman kapsülü: bu yere bırakılmış notu göster
 *  - Mekân hafızası: "Buraya son 4 ay önce geldin · 7. ziyaretin"
 *  - Güvenli varış: gece eve varınca seçili kişiye SMS
 */
object Smart {
    private const val CHANNEL = "smart"

    fun createChannel(c: Context) {
        c.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Hatırlatmalar", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Zaman kapsülü, mekân hafızası, güvenli varış"
            }
        )
    }

    fun onArrival(c: Context, lat: Double, lon: Double, now: Long = System.currentTimeMillis()) {
        val db = LocationDb.get(c)
        try { capsules(c, db, lat, lon, now) } catch (_: Exception) {}
        try { memory(c, db, lat, lon, now) } catch (_: Exception) {}
        try { safeArrival(c, lat, lon, now) } catch (_: Exception) {}
    }

    private fun capsules(c: Context, db: LocationDb, lat: Double, lon: Double, now: Long) {
        for (n in db.capsulesNear(lat, lon, 200.0)) {
            if (now - n.created < 24 * 3600_000L) continue
            val when_ = Instant.ofEpochMilli(n.created).atZone(ZoneId.systemDefault()).toLocalDate()
            notify(c, (n.id % 10_000 + 2000).toInt(), "Zaman kapsülü · ${ago(when_)} bıraktın", n.text)
            db.markDelivered(n.id)
        }
    }

    private fun memory(c: Context, db: LocationDb, lat: Double, lon: Double, now: Long) {
        if (!Prefs.placeMemory(c)) return
        if (Home.near(lat, lon) || Home.nearWork(lat, lon)) return   // her gün gidilen yerlerde susar
        val past = db.near(lat, lon, 150.0).filter { it.t < now - 2 * 3600_000L }
        val visits = Timeline.visits(past)
        val last = visits.lastOrNull() ?: return
        if (now - last.second < 24 * 3600_000L) return
        val lastDay = Instant.ofEpochMilli(last.second).atZone(ZoneId.systemDefault()).toLocalDate()
        val note = db.notesNear(lat, lon, 150.0).firstOrNull { !it.capsule }
        val text = "Buraya son ${ago(lastDay)} geldin · ${visits.size + 1}. ziyaretin" + (note?.let { "\nNotun: ${it.text}" } ?: "")
        notify(c, 1999, "Tekrar hoş geldin", text)
    }

    private fun safeArrival(c: Context, lat: Double, lon: Double, now: Long) {
        val phone = Prefs.safePhone(c).trim()
        if (phone.isEmpty() || !Home.near(lat, lon)) return
        val z = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
        val from = Prefs.safeFromHour(c)
        if (!(z.hour >= from || z.hour < 6)) return
        // Gece yarısından sonra varış bir önceki geceye sayılır
        val night = (if (z.hour < 6) z.toLocalDate().minusDays(1) else z.toLocalDate()).toEpochDay()
        if (Prefs.safeLastDay(c) == night) return
        val msg = "Eve vardım (%02d:%02d)".format(z.hour, z.minute)
        if (ContextCompat.checkSelfPermission(c, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) {
            val sms = if (Build.VERSION.SDK_INT >= 31) c.getSystemService(SmsManager::class.java) else @Suppress("DEPRECATION") SmsManager.getDefault()
            sms.sendTextMessage(phone, null, msg, null, null)
            Prefs.setSafeLastDay(c, night)
            notify(c, 1998, "Güvenli varış", "$phone numarasına \"$msg\" gönderildi")
        } else {
            notify(c, 1998, "Eve vardın", "SMS izni olmadığı için mesaj gönderilemedi")
        }
        LocationDb.get(c).logEvent("safe_sms")
    }

    private fun ago(d: LocalDate): String {
        val days = ChronoUnit.DAYS.between(d, LocalDate.now())
        return when {
            days <= 1 -> "dün"
            days < 30 -> "$days gün önce"
            days < 365 -> "${days / 30} ay önce"
            else -> "${days / 365} yıl önce"
        }
    }

    private fun notify(c: Context, id: Int, title: String, text: String) {
        val open = PendingIntent.getActivity(c, id, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true).build()
        try { c.getSystemService(NotificationManager::class.java).notify(id, n) } catch (_: SecurityException) {}
    }
}
