package com.pixel.notiwidget.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log
import com.pixel.notiwidget.data.WidgetPreferences

/**
 * Lightweight started service (no foreground notification) that keeps the process
 * out of Android's cached-app freezer while lockscreen privacy tracking is enabled,
 * ensuring ACTION_SCREEN_OFF / ACTION_SCREEN_ON / ACTION_USER_PRESENT broadcasts arrive.
 */
class LockStateKeepAliveService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    companion object {
        private const val TAG = "LockStateKeepAliveSvc"

        fun sync(context: Context) {
            val intent = Intent(context, LockStateKeepAliveService::class.java)
            if (WidgetPreferences.hideContentWhenLocked(context)) {
                runCatching { context.startService(intent) }
                    .onFailure { err ->
                        Log.w(TAG, "No se pudo iniciar LockStateKeepAliveService: ${err.message}")
                    }
            } else {
                runCatching { context.stopService(intent) }
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, LockStateKeepAliveService::class.java))
            }
        }
    }
}
