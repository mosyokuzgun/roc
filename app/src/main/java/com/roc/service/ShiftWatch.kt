package com.roc.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.roc.R
import com.roc.data.*
import com.roc.ui.L
import com.roc.ui.MainActivity
import com.roc.ui.daySegs
import com.roc.ui.fmtDuration
import com.roc.ui.fmtMinute
import com.roc.ui.fmtTime
import java.time.LocalDate
import java.time.LocalTime

/**
 * Mesai defteri soruları:
 *  - Normal bitişten 15 dk sonra hâlâ İş'teysen: "Mesai devam ediyor mu?"
 *  - Devam ediyorsa: "Mesaiyi bitir" tuşlu bildirim
 *  - Eve varınca fazla mesai 15 dk'yı geçtiyse: "Neden?" (yazarak ya da hazır seçenekle)
 */
object ShiftWatch {
    private const val CH = "smart"
    private const val N_ASK = 3101; private const val N_OPEN = 3102; private const val N_REASON = 3103
    const val ACT_END_NORMAL = "com.roc.shift.END_NORMAL"
    const val ACT_CONTINUE = "com.roc.shift.CONTINUE"
    const val ACT_END_NOW = "com.roc.shift.END_NOW"
    const val ACT_REASON = "com.roc.shift.REASON"
    const val KEY_REASON = "reason"

    private fun today() = LocalDate.now()

    /** Her konum kaydında çağrılır (hafif: sadece tercih okur). */
    fun onLocation(c: Context, lat: Double, lon: Double) {
        if (!Prefs.shiftAsk(c) || Home.work == null) return
        val d = today()
        if (!Work.isWorkday(c, d) || Prefs.dayFlag(c, "shiftAsked") == d.toEpochDay()) return
        val m = LocalTime.now().let { it.hour * 60 + it.minute }
        if (m < Prefs.workEndMin(c) + 15 || !Home.nearWork(lat, lon)) return
        Prefs.setDayFlag(c, "shiftAsked", d.toEpochDay())
        val end = fmtMinute(Prefs.workEndMin(c))
        notify(c, N_ASK, NotificationCompat.Builder(c, CH).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(L("Mesai devam ediyor mu?"))
            .setContentText(L("Normal bitiş %1\$s. Hâlâ İş'tesin.", end))
            .setContentIntent(open(c))
            .addAction(0, L("Hayır, %1\$s'de bitti", end), act(c, ACT_END_NORMAL))
            .addAction(0, L("Evet, devam"), act(c, ACT_CONTINUE))
            .setAutoCancel(true))
    }

    /** Eve varınca: fazla mesainin nedeni. */
    fun onHome(c: Context) {
        if (!Prefs.shiftAsk(c) || Home.work == null) return
        val d = today()
        if (Prefs.dayFlag(c, "reasonAsked") == d.toEpochDay()) return
        val db = LocationDb.get(c)
        val wd = Work.build(c, d, daySegs(db, d).second, db.shift(d.toEpochDay())) ?: return
        cancel(c, N_OPEN)
        if (wd.overtimeMs < 15 * 60_000L || wd.reason.isNotEmpty()) return
        Prefs.setDayFlag(c, "reasonAsked", d.toEpochDay())
        val input = RemoteInput.Builder(KEY_REASON).setLabel(L("Neden?")).build()
        val write = NotificationCompat.Action.Builder(0, L("Yaz"), act(c, ACT_REASON, mutable = true)).addRemoteInput(input).build()
        val b = NotificationCompat.Builder(c, CH).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(L("Bugün %1\$s fazla mesai", fmtDuration(wd.overtimeMs)))
            .setContentText(L("Neden kaldın? Mesai defterine not edilir."))
            .setContentIntent(open(c)).addAction(write).setAutoCancel(true)
        val presets = (db.recentReasons(2) + listOf(L("Yoğunluk"), L("Toplantı"))).distinct().take(2)
        presets.forEachIndexed { i, r -> b.addAction(0, r, act(c, ACT_REASON, extra = r, code = i + 1)) }
        notify(c, N_REASON, b)
    }

    internal fun handle(c: Context, i: Intent) {
        val db = LocationDb.get(c)
        val d = today(); val day = d.toEpochDay()
        val cur = db.shift(day) ?: Shift(day)
        when (i.action) {
            ACT_END_NORMAL -> { db.putShift(cur.copy(end = Work.at(d, Prefs.workEndMin(c)), confirmed = true)); cancel(c, N_ASK) }
            ACT_CONTINUE -> {
                cancel(c, N_ASK)
                notify(c, N_OPEN, NotificationCompat.Builder(c, CH).setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle(L("Fazla mesai sürüyor"))
                    .setContentText(L("İşin bitince dokun; çıkış saatin ayrıca kaydedilir."))
                    .setOngoing(true).setContentIntent(open(c))
                    .addAction(0, L("Mesaiyi bitir"), act(c, ACT_END_NOW)))
            }
            ACT_END_NOW -> { db.putShift(cur.copy(end = System.currentTimeMillis(), confirmed = true)); cancel(c, N_OPEN) }
            ACT_REASON -> {
                val r = i.getStringExtra("value") ?: RemoteInput.getResultsFromIntent(i)?.getCharSequence(KEY_REASON)?.toString()
                if (!r.isNullOrBlank()) db.putShift(cur.copy(reason = r.trim()))
                cancel(c, N_REASON)
            }
        }
    }

    private fun act(c: Context, a: String, extra: String? = null, code: Int = 0, mutable: Boolean = false): PendingIntent {
        val i = Intent(c, ShiftReceiver::class.java).setAction(a).also { if (extra != null) it.putExtra("value", extra) }
        val f = PendingIntent.FLAG_UPDATE_CURRENT or (if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE)
        return PendingIntent.getBroadcast(c, a.hashCode() + code, i, f)
    }

    private fun open(c: Context) = PendingIntent.getActivity(c, 3100,
        Intent(c, MainActivity::class.java).putExtra(NavBus.EXTRA_PAGE, 7)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun notify(c: Context, id: Int, b: NotificationCompat.Builder) {
        try { c.getSystemService(NotificationManager::class.java).notify(id, b.build()) } catch (_: SecurityException) {}
    }
    private fun cancel(c: Context, id: Int) = c.getSystemService(NotificationManager::class.java).cancel(id)
}

class ShiftReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val pr = goAsync()
        Thread { try { ShiftWatch.handle(c, i) } finally { pr.finish() } }.start()
    }
}
