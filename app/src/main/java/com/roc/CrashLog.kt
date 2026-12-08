package com.roc

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.LocalDateTime

/** Çökmeleri dosyaya yazar; bir sonraki açılışta kullanıcıya gösterilir. */
object CrashLog {
    private fun file(c: Context) = File(c.filesDir, "crash.txt")

    fun install(c: Context) {
        val app = c.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { record(app, "Çökme (${t.name})", e) } catch (_: Throwable) {}
            prev?.uncaughtException(t, e)
        }
    }

    fun record(c: Context, title: String, e: Throwable) {
        val sw = StringWriter()
        e.printStackTrace(PrintWriter(sw))
        val text = buildString {
            append("$title · ${LocalDateTime.now()}\n")
            append("Sürüm: ${BuildInfo.VERSION} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}\n\n")
            append(sw.toString().take(12_000))
        }
        file(c).appendText(text + "\n\n")
    }

    /**
     * Android 11+: sistemin kaydettiği son çıkış nedenlerine bakar. Java'nın yakalayamadığı
     * yerel kod çökmelerini (ör. harita motoru) ve donmaları (ANR) da rapora ekler.
     */
    fun checkExitReasons(c: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        try {
            val sp = c.getSharedPreferences("crashlog", Context.MODE_PRIVATE)
            val last = sp.getLong("lastExitCheck", 0)
            val am = c.getSystemService(android.app.ActivityManager::class.java)
            val infos = am.getHistoricalProcessExitReasons(c.packageName, 0, 5)
            var newest = last
            for (i in infos) {
                if (i.timestamp <= last) continue
                newest = maxOf(newest, i.timestamp)
                val kind = when (i.reason) {
                    android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "Yerel kod çökmesi"
                    android.app.ApplicationExitInfo.REASON_ANR -> "Donma (ANR)"
                    else -> continue
                }
                val trace = try {
                    i.traceInputStream?.use { s ->
                        val bytes = s.readNBytesCompat(256 * 1024)
                        if (i.reason == android.app.ApplicationExitInfo.REASON_ANR) String(bytes).take(6000)
                        else printable(bytes)
                    }
                } catch (_: Exception) { null }
                val text = buildString {
                    append("$kind · ${java.time.Instant.ofEpochMilli(i.timestamp)}\n")
                    append("Sürüm: ${BuildInfo.VERSION} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}\n")
                    i.description?.let { append("Açıklama: $it\n") }
                    if (!trace.isNullOrBlank()) append("\n").append(trace)
                }
                file(c).appendText(text + "\n\n")
            }
            sp.edit().putLong("lastExitCheck", newest).apply()
        } catch (_: Throwable) {}
    }

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() < max) { val n = read(buf); if (n < 0) break; out.write(buf, 0, n) }
        return out.toByteArray()
    }

    /** Tombstone ikili (protobuf) gelir; içinden okunabilir satırları (kütüphane, fonksiyon, sinyal) çıkar. */
    private fun printable(b: ByteArray): String {
        val runs = ArrayList<String>()
        val sb = StringBuilder()
        for (x in b) {
            val ch = x.toInt() and 0xff
            if (ch in 32..126) sb.append(ch.toChar()) else { if (sb.length >= 6) runs.add(sb.toString()); sb.setLength(0) }
        }
        val keep = runs.filter { r -> listOf(".so", "SIG", "Abort", "abort", "Exception", "maplibre", "mbgl", "Fatal", "signal").any { r.contains(it) } }
        return keep.distinct().take(60).joinToString("\n")
    }

    fun read(c: Context): String? = file(c).takeIf { it.exists() && it.length() > 0 }?.readText()
    fun clear(c: Context) { file(c).delete() }
}

object BuildInfo { const val VERSION = "1.29" }
