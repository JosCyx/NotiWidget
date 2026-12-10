package com.pixel.notiwidget

import android.app.Application
import com.pixel.notiwidget.util.AppErrorLogger

class NotiWidgetApp : Application() {

    override fun onCreate() {
        super.onCreate()
        AppErrorLogger.init(this)
        AppErrorLogger.installCrashHandler(this)
    }
}
