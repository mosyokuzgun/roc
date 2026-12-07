package com.roc

import android.app.Application
import com.roc.service.TrackingService

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        CrashLog.checkExitReasons(this)
        TrackingService.createChannel(this)
        com.roc.service.SummaryNotifier.createChannel(this)
        com.roc.service.SummaryNotifier.schedule(this)
    }
}
