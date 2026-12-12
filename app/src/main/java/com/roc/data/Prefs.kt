package com.roc.data

import com.roc.ui.L

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("konum", Context.MODE_PRIVATE)

    fun tracking(c: Context) = sp(c).getBoolean("tracking", false)
    fun setTracking(c: Context, v: Boolean) = sp(c).edit().putBoolean("tracking", v).apply()

    /** Akıllı pil modu: sabitken seyrek, hareket halindeyken sık kayıt. */
    fun smart(c: Context) = sp(c).getBoolean("smart", true)
    fun setSmart(c: Context, v: Boolean) = sp(c).edit().putBoolean("smart", v).apply()

    fun movingSec(c: Context) = sp(c).getInt("movingSec", 15)
    fun setMovingSec(c: Context, v: Int) = sp(c).edit().putInt("movingSec", v).apply()

    fun stillMin(c: Context) = sp(c).getInt("stillMin", 5)
    fun setStillMin(c: Context, v: Int) = sp(c).edit().putInt("stillMin", v).apply()

    // ---- Uygulama kilidi ----
    fun lockEnabled(c: Context) = sp(c).getBoolean("lock", true)
    /** system | light | dark */
    fun themeMode(c: Context) = sp(c).getString("theme", "system") ?: "system"
    fun setThemeMode(c: Context, v: String) = sp(c).edit().putString("theme", v).apply()
    // Mesai
    fun workStartMin(c: Context) = sp(c).getInt("workStart", 9 * 60)
    fun setWorkStartMin(c: Context, v: Int) = sp(c).edit().putInt("workStart", v).apply()
    fun workEndMin(c: Context) = sp(c).getInt("workEnd", 18 * 60)
    fun setWorkEndMin(c: Context, v: Int) = sp(c).edit().putInt("workEnd", v).apply()
    /** Pzt=bit0 … Paz=bit6 */
    fun workDays(c: Context) = sp(c).getInt("workDays", 0b0011111)
    fun setWorkDays(c: Context, v: Int) = sp(c).edit().putInt("workDays", v).apply()
    fun shiftAsk(c: Context) = sp(c).getBoolean("shiftAsk", true)
    fun setShiftAsk(c: Context, v: Boolean) = sp(c).edit().putBoolean("shiftAsk", v).apply()
    fun dayFlag(c: Context, k: String) = sp(c).getLong(k, -1)
    fun setDayFlag(c: Context, k: String, v: Long) = sp(c).edit().putLong(k, v).apply()
    fun dynamicColor(c: Context) = sp(c).getBoolean("dynamicColor", false)
    fun setDynamicColor(c: Context, v: Boolean) = sp(c).edit().putBoolean("dynamicColor", v).apply()
    fun onboarded(c: Context) = sp(c).getBoolean("onboarded", false)
    fun setOnboarded(c: Context, v: Boolean) = sp(c).edit().putBoolean("onboarded", v).apply()
    fun miles(c: Context) = sp(c).getBoolean("miles", false)
    fun setMiles(c: Context, v: Boolean) = sp(c).edit().putBoolean("miles", v).apply()
    fun geocode(c: Context) = sp(c).getBoolean("geocode", true)
    fun setGeocode(c: Context, v: Boolean) = sp(c).edit().putBoolean("geocode", v).apply()
    fun setLockEnabled(c: Context, v: Boolean) = sp(c).edit().putBoolean("lock", v).apply()

    /** Arka plandan dönüşte kilidin devreye gireceği süre (sn). 0 = hemen. */
    fun lockAfterSec(c: Context) = sp(c).getInt("lockAfter", 0)
    fun setLockAfterSec(c: Context, v: Int) = sp(c).edit().putInt("lockAfter", v).apply()

    // ---- Akıllı özellikler ----
    /** Bir yere varınca önceki ziyaretleri hatırlat. */
    fun placeMemory(c: Context) = sp(c).getBoolean("placeMemory", true)
    fun setPlaceMemory(c: Context, v: Boolean) = sp(c).edit().putBoolean("placeMemory", v).apply()

    /** Gece eve varınca seçili kişiye SMS. Boş = kapalı. */
    fun safePhone(c: Context) = sp(c).getString("safePhone", "") ?: ""
    fun setSafePhone(c: Context, v: String) = sp(c).edit().putString("safePhone", v).apply()
    /** whatsapp | sms | telegram */
    fun safeChannel(c: Context) = sp(c).getString("safeChannel", "whatsapp") ?: "whatsapp"
    fun setSafeChannel(c: Context, v: String) = sp(c).edit().putString("safeChannel", v).apply()
    /** Güvenli varış başlangıç saati (gün içindeki dakika); sabah 6'ya kadar geçerli. */
    fun safeFromMin(c: Context) = sp(c).getInt("safeFromMin", sp(c).getInt("safeFrom", 21) * 60)
    fun setSafeFromMin(c: Context, v: Int) = sp(c).edit().putInt("safeFromMin", v).apply()
    fun safeArrive(c: Context) = sp(c).getBoolean("safeArrive", true)
    fun setSafeArrive(c: Context, v: Boolean) = sp(c).edit().putBoolean("safeArrive", v).apply()
    fun safeToMin(c: Context) = sp(c).getInt("safeToMin", 6 * 60)
    fun setSafeToMin(c: Context, v: Int) = sp(c).edit().putInt("safeToMin", v).apply()
    fun departFromMin(c: Context) = sp(c).getInt("departFromMin", 18 * 60)
    fun setDepartFromMin(c: Context, v: Int) = sp(c).edit().putInt("departFromMin", v).apply()
    fun departToMin(c: Context) = sp(c).getInt("departToMin", 6 * 60)
    fun setDepartToMin(c: Context, v: Int) = sp(c).edit().putInt("departToMin", v).apply()
    fun safeDepart(c: Context) = sp(c).getBoolean("safeDepart", false)
    fun setSafeDepart(c: Context, v: Boolean) = sp(c).edit().putBoolean("safeDepart", v).apply()
    fun safeDepartLast(c: Context) = sp(c).getLong("safeDepartLast", -1)
    fun setSafeDepartLast(c: Context, v: Long) = sp(c).edit().putLong("safeDepartLast", v).apply()
    fun safeLastDay(c: Context) = sp(c).getLong("safeLast", -1)
    fun setSafeLastDay(c: Context, v: Long) = sp(c).edit().putLong("safeLast", v).apply()

    fun steps(c: Context) = sp(c).getBoolean("steps", false)
    fun setSteps(c: Context, v: Boolean) = sp(c).edit().putBoolean("steps", v).apply()
    fun stepLast(c: Context) = sp(c).getFloat("stepLast", -1f)
    fun setStepLast(c: Context, v: Float) = sp(c).edit().putFloat("stepLast", v).apply()

    // ---- Bildirimler ----
    /** Kalıcı kayıt bildiriminde bugünün özeti (km, durum). */
    fun notifDetail(c: Context) = sp(c).getBoolean("notifDetail", true)
    fun setNotifDetail(c: Context, v: Boolean) = sp(c).edit().putBoolean("notifDetail", v).apply()

    fun dailySummary(c: Context) = sp(c).getBoolean("dailySummary", false)
    fun setDailySummary(c: Context, v: Boolean) = sp(c).edit().putBoolean("dailySummary", v).apply()

    fun weeklySummary(c: Context) = sp(c).getBoolean("weeklySummary", false)
    fun setWeeklySummary(c: Context, v: Boolean) = sp(c).edit().putBoolean("weeklySummary", v).apply()

    /** Özet bildirim saati (gün içi dakika). */
    fun summaryMinute(c: Context) = sp(c).getInt("summaryMinute", 21 * 60)
    fun setSummaryMinute(c: Context, v: Int) = sp(c).edit().putInt("summaryMinute", v).apply()

    /** Konum uzun süre alınamazsa uyar. */
    fun warnNoFix(c: Context) = sp(c).getBoolean("warnNoFix", true)
    fun setWarnNoFix(c: Context, v: Boolean) = sp(c).edit().putBoolean("warnNoFix", v).apply()
}

/** Servis ile arayüz arasındaki canlı durum. */
object TrackingState {
    val running = MutableStateFlow(false)
    val moving = MutableStateFlow(true)
    val lastFix = MutableStateFlow(0L)
}

/** Sekmeler arası L("şu güne git") isteği. */
object NavBus {
    val openDay = MutableStateFlow<java.time.LocalDate?>(null)
    /** Analiz'de açılacak detay sayfası (0 Bugün, 1 Bu hafta …) */
    val openAnalysis = MutableStateFlow<Int?>(null)
    const val EXTRA_PAGE = "open_analysis_page"
}
