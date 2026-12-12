package com.roc.data

import android.content.Context
import java.time.LocalDate
import java.time.ZoneId

/** Kullanıcının mesai kaydı. start/end null ise konumdan gelen saat kullanılır. */
data class Shift(
    val day: Long, val start: Long? = null, val end: Long? = null, val breakMin: Int = 0,
    val reason: String = "", val note: String = "", val confirmed: Boolean = false, val manual: Boolean = false,
)

/** Defterdeki bir gün: konumdan görülen ve mesai olarak sayılan saatler. */
data class WorkDay(
    val date: LocalDate,
    val presentFrom: Long?, val presentTo: Long?,     // konum: İş'te bulunma
    val start: Long?, val end: Long?,                 // mesai (düzeltilmiş ya da konumdan)
    val breakMin: Int, val netMs: Long, val overtimeMs: Long,
    val reason: String, val note: String,
    val edited: Boolean, val confirmed: Boolean, val manual: Boolean,
)

object Work {
    private val zone get() = ZoneId.systemDefault()
    fun at(date: LocalDate, minute: Int): Long = date.atStartOfDay(zone).toInstant().toEpochMilli() + minute * 60_000L

    fun isWorkday(c: Context, date: LocalDate) = (Prefs.workDays(c) shr (date.dayOfWeek.value - 1)) and 1 == 1

    /** Normal mesai süresi (iş günü değilse 0: tamamı fazla mesai). */
    fun normalMs(c: Context, date: LocalDate): Long =
        if (!isWorkday(c, date)) 0L else ((Prefs.workEndMin(c) - Prefs.workStartMin(c)).coerceAtLeast(0)) * 60_000L

    /** İş'te geçen duraklardan bulunma aralığı. */
    fun presence(segs: List<Seg>): Pair<Long, Long>? {
        val w = segs.filterIsInstance<Seg.Stay>().filter { Home.nearWork(it.stop.lat, it.stop.lon) }
        return if (w.isEmpty()) null else w.first().start to w.last().end
    }

    fun build(c: Context, date: LocalDate, segs: List<Seg>, s: Shift?): WorkDay? {
        val p = presence(segs)
        if (p == null && s == null) return null
        val start = s?.start ?: p?.first
        val end = s?.end ?: p?.second
        val brk = s?.breakMin ?: 0
        val net = if (start != null && end != null) (end - start - brk * 60_000L).coerceAtLeast(0) else 0L
        val ot = (net - normalMs(c, date)).coerceAtLeast(0)
        return WorkDay(date, p?.first, p?.second, start, end, brk, net, ot, s?.reason ?: "", s?.note ?: "",
            edited = s != null && (s.start != null || s.end != null), confirmed = s?.confirmed == true, manual = s?.manual == true)
    }
}
