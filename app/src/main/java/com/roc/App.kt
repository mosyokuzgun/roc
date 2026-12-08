package com.roc

import android.app.Application
import com.roc.service.TrackingService

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        com.roc.ui.Units.miles = com.roc.data.Prefs.miles(this)
        CrashLog.checkExitReasons(this)
        TrackingService.createChannel(this)
        com.roc.service.SummaryNotifier.createChannel(this)
        com.roc.service.SummaryNotifier.schedule(this)
    }
}
