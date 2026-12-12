package com.roc.service

import com.roc.ui.L

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.roc.R
import com.roc.data.LocationDb
import com.roc.data.Prefs
import com.roc.data.Stats
import com.roc.data.Timeline
import com.roc.data.Seg
import com.roc.data.match
import com.roc.ui.MainActivity
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Günlük ve haftalık özet bildirimleri (AlarmManager ile, kesin alarm izni gerekmez). */
class SummaryNotifier : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try {
                when (intent.action) {
                    ACTION_DAILY -> if (Prefs.dailySummary(context)) postDaily(context)
                    ACTION_WEEKLY -> if (Prefs.weeklySummary(context)) postWeekly(context)
                }
                schedule(context)
            } finally {
                pending.finish()
            }
        }.start()
    }

    companion object {
        const val ACTION_DAILY = "com.roc.DAILY_SUMMARY"
        const val ACTION_WEEKLY = "com.roc.WEEKLY_SUMMARY"
        const val CHANNEL = "summary"
        private val TR get() = Locale.getDefault()

        fun createChannel(c: Context) {
            c.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, L("Özetler"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = L("Günlük ve haftalık hareket özeti")
                }
            )
        }

        private fun ms(d: LocalDate) = d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

        private fun km(m: Double) =
            if (m < 1000) "${m.toInt()} m" else String.format(TR, "%.1f km", m / 1000)

        private fun dur(ms: Long): String {
            val min = ms / 60_000; val h = min / 60
            return if (h > 0) "$h sa ${min % 60} dk" else "$min dk"
        }

        fun dailyText(c: Context, day: LocalDate = LocalDate.now()): String {
            val db = LocationDb.get(c)
            val pts = db.between(ms(day), ms(day.plusDays(1)))
            if (pts.isEmpty()) return L("Bugün kayıt yok.")
            val segs = Timeline.build(pts)
            val stays = segs.filterIsInstance<Seg.Stay>()
            val places = db.places()
            val longest = stays.maxByOrNull { it.stop.durationMs }
            val sb = StringBuilder(L("%1\$s yol, %2\$s durak", km(Stats.pathDistance(pts)), stays.size))
            if (longest != null) {
                val name = places.match(longest.stop.lat, longest.stop.lon)?.name
                sb.append(L(". En uzun durak"))
                if (name != null) sb.append(": $name")
                sb.append(" (${dur(longest.stop.durationMs)})")
            }
            return sb.append('.').toString()
        }

        fun weeklyText(c: Context): String {
            val db = LocationDb.get(c)
            val start = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val end = start.plusDays(7)
            val dist = (0 until 7).sumOf { i ->
                val d = start.plusDays(i.toLong())
                Stats.pathDistance(db.between(ms(d), ms(d.plusDays(1))))
            }
            val newPlaces = db.newPlaces(ms(start), ms(end))
            return L("Bu hafta %1\$s yol, %2\$s yeni yer.", km(dist), newPlaces)
        }

        private fun post(c: Context, id: Int, title: String, text: String, page: Int) {
            val open = PendingIntent.getActivity(
                c, id, Intent(c, MainActivity::class.java).putExtra(com.roc.data.NavBus.EXTRA_PAGE, page)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val n = NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            try { c.getSystemService(NotificationManager::class.java).notify(id, n) } catch (_: SecurityException) {}
        }

        fun postDaily(c: Context) = post(c, 101, L("Günün özeti"), dailyText(c), 0)
        fun postWeekly(c: Context) = post(c, 102, L("Haftanın özeti"), weeklyText(c), 1)

        /** Açık olan özetler için bir sonraki alarmı kurar (kapalıysa iptal eder). */
        fun schedule(c: Context) {
            val am = c.getSystemService(AlarmManager::class.java)
            val minute = Prefs.summaryMinute(c)
            val now = LocalDateTime.now()
            fun pi(action: String) = PendingIntent.getBroadcast(
                c, action.hashCode(), Intent(c, SummaryNotifier::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            fun at(dt: LocalDateTime) = dt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

            val daily = pi(ACTION_DAILY)
            if (Prefs.dailySummary(c)) {
                var next = now.toLocalDate().atStartOfDay().plusMinutes(minute.toLong())
                if (!next.isAfter(now.plusMinutes(1))) next = next.plusDays(1)
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at(next), daily)
            } else am.cancel(daily)

            val weekly = pi(ACTION_WEEKLY)
            if (Prefs.weeklySummary(c)) {
                var next = now.toLocalDate().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
                    .atStartOfDay().plusMinutes(minute.toLong())
                if (!next.isAfter(now.plusMinutes(1))) next = next.plusWeeks(1)
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at(next), weekly)
            } else am.cancel(weekly)
        }
    }
}
