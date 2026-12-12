package com.roc.service

import com.roc.ui.L

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.HandlerThread
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.roc.R
import com.roc.data.LocationDb
import com.roc.data.Prefs
import com.roc.data.Pt
import com.roc.data.TrackingState
import com.roc.ui.MainActivity
import kotlin.math.max

/**
 * Ön plan servisi. Akıllı modda iki durum arasında geçiş yapar:
 *  - Hareket: yüksek doğruluk, sık kayıt (ör. 15 sn / 10 m)
 *  - Sabit:   dengeli güç, seyrek kayıt (ör. 5 dk). Başka uygulamaların
 *             istediği konumlar da pasif olarak alınır, böylece harekete
 *             geçildiğinde hızla fark edilir.
 * 3 dakika boyunca 75 m'lik bir çemberin dışına çıkılmazsa "sabit" sayılır.
 */
class TrackingService : Service() {

    private lateinit var client: FusedLocationProviderClient
    private lateinit var thread: HandlerThread
    private var started = false
    private var moving = true
    private var anchor: Location? = null
    private var anchorTime = 0L

    private var todayKm = -1.0
    private var lastSummaryAt = 0L
    private val warnCheck = Runnable { checkNoFix() }
    private val handler by lazy { android.os.Handler(thread.looper) }

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach { handle(it) }
            result.lastLocation?.let { l -> try { ShiftWatch.onLocation(this@TrackingService, l.latitude, l.longitude) } catch (_: Exception) {} }
        }

        override fun onLocationAvailability(availability: LocationAvailability) {
            handler.removeCallbacks(warnCheck)
            LocationDb.get(this@TrackingService).logEvent(if (availability.isLocationAvailable) "fix" else "no_fix")
            if (availability.isLocationAvailable) cancelWarning()
            else handler.postDelayed(warnCheck, NO_FIX_WARN_MS)
        }
    }

    /** 15 dk boyunca konum gelmediyse uyar (konum kapalı / GPS yok). */
    private fun checkNoFix() {
        if (!Prefs.warnNoFix(this)) return
        if (System.currentTimeMillis() - TrackingState.lastFix.value < NO_FIX_WARN_MS) return
        val open = PendingIntent.getActivity(
            this, 2, Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(this, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(L("Konum alınamıyor"))
            .setContentText(L("15 dakikadır konum gelmiyor. Konum servisleri kapalı olabilir."))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try { getSystemService(NotificationManager::class.java).notify(WARN_ID, n) } catch (_: SecurityException) {}
    }

    private fun cancelWarning() = getSystemService(NotificationManager::class.java).cancel(WARN_ID)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        client = LocationServices.getFusedLocationProviderClient(this)
        thread = HandlerThread("konum").also { it.start() }
        createChannel(this)
        Smart.createChannel(this)
        handler.post {
            try { com.roc.data.Home.load(this, LocationDb.get(this)) } catch (_: Exception) {}
            LocationDb.get(this).logEvent("start")
        }
        startSteps()
    }

    // ---- Adım sayacı (telefonun donanım sayacı; açılıştan beri toplam verir) ----
    private var stepListener: android.hardware.SensorEventListener? = null

    private fun startSteps() {
        if (!Prefs.steps(this)) return
        if (Build.VERSION.SDK_INT >= 29 && ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) return
        val sm = getSystemService(android.hardware.SensorManager::class.java) ?: return
        val sensor = sm.getDefaultSensor(android.hardware.Sensor.TYPE_STEP_COUNTER) ?: return
        val l = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(e: android.hardware.SensorEvent) {
                val total = e.values[0]
                val last = Prefs.stepLast(this@TrackingService)
                val delta = when { last < 0 -> 0f; total >= last -> total - last; else -> total }  // yeniden başlatmada sıfırlanır
                Prefs.setStepLast(this@TrackingService, total)
                if (delta > 0 && delta < 50_000) LocationDb.get(this@TrackingService).addSteps(java.time.LocalDate.now().toEpochDay(), delta.toInt())
            }
            override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) {}
        }
        sm.registerListener(l, sensor, android.hardware.SensorManager.SENSOR_DELAY_NORMAL, 60_000_000, handler)
        stepListener = l
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Prefs.setTracking(this, false)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!hasLocationPermission(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(
                this, NOTIF_ID, buildNotification(),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
            )
        } catch (e: Exception) {
            // Arka plandan başlatma izni yoksa (ör. Android 12+ kısıtları)
            stopSelf()
            return START_NOT_STICKY
        }
        Prefs.setTracking(this, true)
        TrackingState.running.value = true
        if (intent?.action == ACTION_RECONFIGURE) {
            lastSummaryAt = 0L; if (!Prefs.notifDetail(this)) todayKm = -1.0
            stepListener?.let { getSystemService(android.hardware.SensorManager::class.java)?.unregisterListener(it) }; stepListener = null
            startSteps()
        }
        if (!started || intent?.action == ACTION_RECONFIGURE) {
            started = true
            moving = true
            anchor = null
            request()
        }
        return START_STICKY
    }

    private fun request() {
        client.removeLocationUpdates(callback)
        val movingMs = Prefs.movingSec(this) * 1000L
        val req = if (moving || !Prefs.smart(this)) {
            LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, movingMs)
                .setMinUpdateIntervalMillis(movingMs / 2)
                .setMinUpdateDistanceMeters(10f)
                .build()
        } else {
            LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, Prefs.stillMin(this) * 60_000L)
                .setMinUpdateIntervalMillis(movingMs)
                .build()
        }
        try {
            client.requestLocationUpdates(req, callback, thread.looper)
        } catch (e: SecurityException) {
            stopSelf()
        }
        TrackingState.moving.value = moving
        notifyUpdate()
    }

    private fun handle(loc: Location) {
        if (loc.accuracy > 100f) return
        val p = Pt(loc.time, loc.latitude, loc.longitude, loc.accuracy, if (loc.hasSpeed()) loc.speed else 0f)
        LocationDb.get(this).insert(p, if (loc.hasAltitude()) loc.altitude else null)
        TrackingState.lastFix.value = loc.time
        cancelWarning()
        // Bildirimdeki günlük özeti en fazla 5 dk'da bir güncelle
        if (Prefs.notifDetail(this) && System.currentTimeMillis() - lastSummaryAt > 5 * 60_000L) {
            lastSummaryAt = System.currentTimeMillis()
            val start = java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            todayKm = com.roc.data.Stats.pathDistance(LocationDb.get(this).between(start, Long.MAX_VALUE)) / 1000
            notifyUpdate()
        }

        if (!Prefs.smart(this)) return
        val a = anchor
        val threshold = max(STILL_RADIUS, loc.accuracy * 1.5f)
        val fast = loc.hasSpeed() && loc.speed > 2.5f && loc.accuracy <= 50f
        if (a == null || a.distanceTo(loc) > threshold || fast) {
            if (loc.accuracy <= 50f || a == null) {
                anchor = loc
                anchorTime = loc.time
            }
            if (!moving && (fast || a == null || a.distanceTo(loc) > threshold)) {
                moving = true
                request()
                // Bir yerden ayrılındı: akşamsa "Yola çıktım" bildirimi
                (a ?: loc).let { Smart.onDeparture(this, it.latitude, it.longitude) }
            }
        } else if (moving && loc.time - anchorTime > STILL_AFTER_MS) {
            moving = false
            request()
            // Bir yere varıldı: zaman kapsülü, mekân hafızası, güvenli varış
            val a2 = anchor ?: loc
            Smart.onArrival(this, a2.latitude, a2.longitude)
        }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, TrackingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val mode = when {
            !Prefs.smart(this) -> L("Sürekli hassas kayıt")
            moving -> L("Hareket halinde")
            else -> L("Sabit · tasarruf modu")
        }
        val detail = Prefs.notifDetail(this) && todayKm >= 0
        val title = if (detail) String.format(java.util.Locale.getDefault(), L("Bugün %.1f km"), todayKm) else L("Konum kaydediliyor")
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(if (detail) L("Kayıtta · %1\$s", mode) else mode)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, L("Durdur"), stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun notifyUpdate() {
        try {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
        } catch (_: SecurityException) {}
    }

    override fun onDestroy() {
        client.removeLocationUpdates(callback)
        handler.removeCallbacks(warnCheck)
        stepListener?.let { getSystemService(android.hardware.SensorManager::class.java)?.unregisterListener(it) }
        try { LocationDb.get(this).logEvent(if (Prefs.tracking(this)) "killed" else "stop") } catch (_: Exception) {}
        cancelWarning()
        thread.quitSafely()
        TrackingState.running.value = false
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.roc.STOP"
        const val ACTION_RECONFIGURE = "com.roc.RECONFIGURE"
        private const val CHANNEL = "tracking"
        private const val ALERT_CHANNEL = "alerts"
        private const val NOTIF_ID = 7
        private const val WARN_ID = 8
        private const val NO_FIX_WARN_MS = 15 * 60_000L
        private const val STILL_RADIUS = 75f
        private const val STILL_AFTER_MS = 3 * 60_000L

        fun hasLocationPermission(c: Context) =
            ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun hasBackgroundPermission(c: Context) = Build.VERSION.SDK_INT < 29 ||
            ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun start(c: Context, reconfigure: Boolean = false) {
            val i = Intent(c, TrackingService::class.java)
            if (reconfigure) i.action = ACTION_RECONFIGURE
            try { ContextCompat.startForegroundService(c, i) } catch (_: Exception) {}
        }

        fun stop(c: Context) {
            Prefs.setTracking(c, false)
            c.stopService(Intent(c, TrackingService::class.java))
            TrackingState.running.value = false
        }

        fun createChannel(c: Context) {
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, L("Konum kaydı"), NotificationManager.IMPORTANCE_LOW).apply {
                    description = L("Kayıt sürerken gösterilen bildirim")
                    setShowBadge(false)
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(ALERT_CHANNEL, L("Uyarılar"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = L("Konum alınamadığında uyarı")
                }
            )
        }
    }
}
