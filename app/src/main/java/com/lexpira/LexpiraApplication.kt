package com.lexpira

import android.app.Application
import android.content.pm.ApplicationInfo
import com.lexpira.core.common.SafeLogger
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class LexpiraApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        SafeLogger.debugLoggingEnabled = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }
}
