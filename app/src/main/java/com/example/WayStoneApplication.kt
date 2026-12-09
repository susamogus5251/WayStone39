package com.example

import android.app.Application
import com.example.crash.WayStoneCrashReporter

class WayStoneApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        WayStoneCrashReporter.install(this)
    }
}
