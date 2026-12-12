package com.roc.service

import com.roc.ui.L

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
            NotificationChannel(CHANNEL, L("Hatırlatmalar"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = L("Zaman kapsülü, mekân hafızası, güvenli varış")
            }
        )
    }

    fun onArrival(c: Context, lat: Double, lon: Double, now: Long = System.currentTimeMillis()) {
        val db = LocationDb.get(c)
        try { capsules(c, db, lat, lon, now) } catch (_: Exception) {}
        try { safeArrival(c, lat, lon, now) } catch (_: Exception) {}
        try { if (Home.near(lat, lon)) ShiftWatch.onHome(c) } catch (_: Exception) {}
    }

    private fun capsules(c: Context, db: LocationDb, lat: Double, lon: Double, now: Long) {
        for (n in db.capsulesNear(lat, lon, 200.0)) {
            if (now - n.created < 24 * 3600_000L) continue
            val when_ = Instant.ofEpochMilli(n.created).atZone(ZoneId.systemDefault()).toLocalDate()
            val place = com.roc.ui.knownName(lat, lon, db.places()) ?: n.label
            notify(c, (n.id % 10_000 + 2000).toInt(),
                (place?.let { "$it · " } ?: "") + L("%1\$s bıraktığın not", ago(when_)), n.text)
            db.markDelivered(n.id)
        }
    }

    private fun memory(c: Context, db: LocationDb, lat: Double, lon: Double, now: Long) {
        if (!Prefs.placeMemory(c)) return
        if (Home.near(lat, lon) || Home.nearWork(lat, lon)) return   // her gün gidilen yerlerde susar
        val past = db.near(lat, lon, 150.0).filter { it.t < now - 2 * 3600_000L }
        val visits = Timeline.visits(past)
        val last = visits.lastOrNull() ?: return
        val note = db.notesNear(lat, lon, 150.0).firstOrNull { !it.capsule }
        val name = com.roc.ui.knownName(lat, lon, db.places())
        // Benzinlik, market gibi kısa uğrak yerlerinde susar: notu ya da adı yoksa
        // en az bir kez 30 dk'dan uzun kalınmış ve son gelişin üzerinden 2 hafta geçmiş olmalı
        if (note == null && name == null) {
            if (visits.none { it.second - it.first >= 30 * 60_000L }) return
            if (now - last.second < 14 * 24 * 3600_000L) return
            if (visits.size > 15) return
        } else if (now - last.second < 24 * 3600_000L) return
        val lastDay = Instant.ofEpochMilli(last.second).atZone(ZoneId.systemDefault()).toLocalDate()
        val place = name ?: com.roc.ui.shortAddress(c, lat, lon)
        val title = if (place != null) L("Tekrar hoş geldin · %1\$s", place) else L("Tekrar hoş geldin")
        val text = L("Buraya son %1\$s geldin · %2\$s. ziyaretin", ago(lastDay), visits.size + 1) + (note?.let { "\n" + L("Notun: ") + it.text } ?: "")
        notify(c, 1999, title, text)
    }

    /** Saat aralığında mı? Aralık gece yarısını aşabilir (ör. 21:00–06:00); o zaman sabahki kısım önceki güne sayılır. */
    internal fun windowDay(now: Long, from: Int, to: Int): Long? {
        val z = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
        val m = z.hour * 60 + z.minute
        val inside = if (from <= to) m in from until to else (m >= from || m < to)
        if (!inside) return null
        return (if (from > to && m < to) z.toLocalDate().minusDays(1) else z.toLocalDate()).toEpochDay()
    }

    private fun safeArrival(c: Context, lat: Double, lon: Double, now: Long) {
        val phone = Prefs.safePhone(c).trim()
        if (phone.isEmpty() || !Prefs.safeArrive(c) || !Home.near(lat, lon)) return
        val night = windowDay(now, Prefs.safeFromMin(c), Prefs.safeToMin(c)) ?: return
        if (Prefs.safeLastDay(c) == night) return
        val z = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
        postSend(c, 1998, L("Eve vardın"), L("Eve vardım (%02d:%02d)").format(z.hour, z.minute))
        Prefs.setSafeLastDay(c, night)
        LocationDb.get(c).logEvent("safe_sms")
    }

    /** Akşam bir yerden (ev dışı) ayrılınca "Yola çıktım" bildirimi. */
    fun onDeparture(c: Context, lat: Double, lon: Double) {
        try {
            val phone = Prefs.safePhone(c).trim()
            if (phone.isEmpty() || !Prefs.safeDepart(c) || Home.near(lat, lon)) return
            val now = System.currentTimeMillis()
            val night = windowDay(now, Prefs.departFromMin(c), Prefs.departToMin(c)) ?: return
            if (Prefs.safeDepartLast(c) == night) return
            val z = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
            postSend(c, 1996, L("Yola çıktın"), L("Yola çıktım (%02d:%02d)").format(z.hour, z.minute))
            Prefs.setSafeDepartLast(c, night)
        } catch (e: Exception) { com.roc.CrashLog.record(c, "Çıkış bildirimi", e) }
    }

    /** İzin yok, otomatik gönderme yok: bildirimdeki tuş seçilen uygulamayı hazır metinle açar. */
    private fun postSend(c: Context, id: Int, title: String, msg: String) {
        val ch = Prefs.safeChannel(c)
        val pi = PendingIntent.getActivity(c, id, sendIntent(c, ch, Prefs.safePhone(c).trim(), msg), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val label = when (ch) { "sms" -> L("SMS ile bildir"); "telegram" -> L("Telegram ile bildir"); else -> L("WhatsApp ile bildir") }
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat).setContentTitle(title)
            .setContentText(L("Haber vermek için dokun: \"%1\$s\"", msg))
            .setContentIntent(pi).addAction(0, label, pi)
            .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).build()
        try { c.getSystemService(NotificationManager::class.java).notify(id, n) } catch (_: SecurityException) {}
    }

    fun sendIntent(c: Context, ch: String, phone: String, msg: String): Intent {
        val digits = phone.filter { it.isDigit() }
        val i = when (ch) {
            "sms" -> Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("smsto:" + phone.filter { it.isDigit() || it == '+' }))
                .putExtra("sms_body", msg)
            "telegram" -> Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, msg).setPackage("org.telegram.messenger")
            else -> Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://wa.me/$digits?text=" + android.net.Uri.encode(msg)))
        }
        val ok = i.resolveActivity(c.packageManager) != null
        return (if (ok) i else Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, msg), null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun ago(d: LocalDate): String {
        val days = ChronoUnit.DAYS.between(d, LocalDate.now())
        return when {
            days <= 1 -> L("dün")
            days < 30 -> L("%1\$s gün önce", days)
            days < 365 -> L("%1\$s ay önce", days / 30)
            else -> L("%1\$s yıl önce", days / 365)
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
