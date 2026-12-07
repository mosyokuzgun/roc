package com.roc.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.roc.data.Prefs

/** Telefon yeniden açıldığında (veya uygulama güncellendiğinde) kaydı sürdürür. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        SummaryNotifier.schedule(context)
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) try { com.roc.data.LocationDb.get(context).logEvent("boot") } catch (_: Exception) {}
        if (Prefs.tracking(context) &&
            TrackingService.hasLocationPermission(context) &&
            TrackingService.hasBackgroundPermission(context)
        ) {
            TrackingService.start(context)
        }
    }
}
